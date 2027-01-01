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
package inetsoft.uql.tabular;

import inetsoft.report.XSessionManager;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.lens.FailedQueryInspector;
import inetsoft.uql.*;
import inetsoft.util.CancelledException;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.Format;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/**
 * This is the base class for defining a tabular query runtime.
 *
 * @version 12.0, 11/15/2013
 * @author InetSoft Technology Corp
 */
public abstract class TabularRuntime {
   /**
    * Execute a tabular query.
    * @param query a tabular query.
    * @param params parameters for query.
    * @return the result of the query.
    */
   public abstract XTableNode runQuery(TabularQuery query, VariableTable params);

   /**
    * Test if the data source is correct (connection). Throws an exception
    * if the data source can be connected.
    */
   public abstract void testDataSource(TabularDataSource<?> ds,
				       VariableTable params) throws Exception;

   /**
    * Gets data source specific meta data.
    *
    * @param mtype                the meta data type.
    * @param dataSource           the data source.
    * @param connectionParameters the connection parameters.
    *
    * @return the requested meta data. The default implementation returns {@code null}.
    *
    * @throws Exception if the meta data could not be obtained.
    */
   @SuppressWarnings("unused")
   public XNode getMetaData(XNode mtype, TabularDataSource<?> dataSource,
                            VariableTable connectionParameters) throws Exception
   {
      return null;
   }

   protected Object transform(TabularQuery query, String header, Object oldValue) {
      final String columnType = query.getColumnType(header);

      if(columnType == null) {
         return oldValue;
      }

      final String formatType = query.getColumnFormat(header);
      final String formatExtent = query.getColumnFormatExtent(header);

      Format fmt = null;

      if(formatType != null) {
         fmt = TableFormat.getFormat(formatType, formatExtent);
      }

      try {
         return Tool.transform(oldValue, columnType, fmt, false);
      }
      catch(Exception e) {
         LOG.debug("Failed to parse number: {}", oldValue, e);
         return null;
      }
   }

   /**
    * Check whether to fill a null value in the variable table with an empty string
    */
   public boolean fillNullVariablesWithEmptyString() {
      return false;
   }

   private static final Logger LOG = LoggerFactory.getLogger(TabularRuntime.class);

   // the pending messages (by identity) that were already there when the current query started
   private static final ThreadLocal<Set<UserMessage>> PENDING_BEFORE_QUERY = new ThreadLocal<>();

   /**
    * Marks the start of a connector query on this thread. A failure of the query is then reported
    * with the newest message recorded after this call, so a message an earlier query left pending
    * is not reported as this query's cause. The returned action ends the mark and restores the
    * enclosing one; call it in a finally block.
    */
   public static Runnable beginQueryMessageScope() {
      Set<UserMessage> previous = PENDING_BEFORE_QUERY.get();
      Set<UserMessage> pending = Collections.newSetFromMap(new IdentityHashMap<>());
      pending.addAll(CoreTool.peekUserMessages());
      PENDING_BEFORE_QUERY.set(pending);

      return () -> {
         if(previous == null) {
            PENDING_BEFORE_QUERY.remove();
         }
         else {
            PENDING_BEFORE_QUERY.set(previous);
         }
      };
   }

   protected XTableNode handleError(VariableTable vars, Throwable e,
                                    Supplier<XTableNode> supplier)
   {
      // the flag is Boolean.TRUE at export time, so a String-only check would turn a scheduled
      // run's query error into an empty table (Bug #78494)
      if(XSessionManager.isScheduler(vars)) {
         throw new RuntimeException("Query failed", e);
      }

      LOG.error("Query failed", e);
      XTableNode node = supplier.get();

      if(node != null) {
         return node;
      }

      if(isCancel(e)) {
         if(isInterruption(e)) {
            Thread.currentThread().interrupt();
         }

         CancelledException cancel = CancelledException.find(e);
         throw cancel != null ? cancel : new CancelledException();
      }

      // A null result here means the query failed, and returning it would show the failure as
      // an empty table. Throw the connector's own message without a cause so it is the text the
      // query layer reports (it reports the deepest cause), as the REST runtime does (Bug #83656).
      throw new RuntimeException(failureMessage(e));
   }

   private static boolean isCancel(Throwable e) {
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(Throwable t = e; t != null && seen.add(t); t = t.getCause()) {
         if(t instanceof InterruptedException || t instanceof CancellationException ||
            t instanceof CancelledException)
         {
            return true;
         }
      }

      return false;
   }

   private static boolean isInterruption(Throwable e) {
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(Throwable t = e; t != null && seen.add(t); t = t.getCause()) {
         if(t instanceof InterruptedException) {
            return true;
         }
      }

      return false;
   }

   private static String failureMessage(Throwable e) {
      String text = latestMessage(CoreTool.peekUserMessages(), PENDING_BEFORE_QUERY.get());

      if(text != null) {
         return text;
      }

      Throwable root = e;
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      while(root.getCause() != null && seen.add(root)) {
         root = root.getCause();
      }

      String rootText = singleLine(FailedQueryInspector.causeMessage(root));
      return "Query failed: " + (rootText != null ? rootText : root.getClass().getSimpleName());
   }

   // the newest pending message the query recorded; outside a query scope every pending message counts
   private static String latestMessage(List<UserMessage> messages, Set<UserMessage> before) {
      for(int i = messages.size() - 1; i >= 0; i--) {
         UserMessage message = messages.get(i);

         if(message == null || (before != null && before.contains(message))) {
            continue;
         }

         String text = singleLine(message.getMessage());

         if(text != null) {
            return text;
         }
      }

      return null;
   }

   // a connector may put its whole request or response into the message (a SQL statement, an
   // HTML error page), which would otherwise reach the chat reply in full
   private static final int MAX_MESSAGE_LENGTH = 500;

   private static String singleLine(String text) {
      if(text == null) {
         return null;
      }

      text = text.replaceAll("\\s*[\\r\\n]+\\s*", " ").trim();

      if(text.isEmpty()) {
         return null;
      }

      return text.length() > MAX_MESSAGE_LENGTH ? text.substring(0, MAX_MESSAGE_LENGTH) + "..." : text;
   }
}
