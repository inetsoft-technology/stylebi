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
package inetsoft.uql.service;

import inetsoft.uql.XDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Holds the registered {@link DataSourceChangeListener}s. Registration is copy-on-write and every
 * call to a listener is guarded: a listener that throws is logged and never affects the change
 * that was notified.
 */
public final class DataSourceChangeListeners {
   private DataSourceChangeListeners() {
   }

   public static void register(DataSourceChangeListener listener) {
      if(listener != null && !LISTENERS.contains(listener)) {
         LISTENERS.add(listener);
      }
   }

   public static void unregister(DataSourceChangeListener listener) {
      LISTENERS.remove(listener);
   }

   /**
    * @return {@code true} if a listener is registered, so that a caller can skip the work of
    *         collecting the arguments.
    */
   public static boolean hasListeners() {
      return !LISTENERS.isEmpty();
   }

   static void fireSaved(String orgId, XDataSource before, XDataSource after) {
      fire("onSaved", l -> l.onSaved(orgId, before, after));
   }

   static void fireRemoved(String orgId, XDataSource removed, String path) {
      fire("onRemoved", l -> l.onRemoved(orgId, removed, path));
   }

   static void fireRenamed(String orgId, XDataSource ds, String oldPath, String newPath) {
      fire("onRenamed", l -> l.onRenamed(orgId, ds, oldPath, newPath));
   }

   static void fireMetadataRefreshed(String orgId, String dxName) {
      fire("onMetadataRefreshed", l -> l.onMetadataRefreshed(orgId, dxName));
   }

   private static void fire(String what, Consumer<DataSourceChangeListener> call) {
      for(DataSourceChangeListener listener : LISTENERS) {
         try {
            call.accept(listener);
         }
         catch(Exception | LinkageError e) {
            LOG.warn("A data source change listener failed in {}", what, e);
         }
      }
   }

   private static final List<DataSourceChangeListener> LISTENERS = new CopyOnWriteArrayList<>();
   private static final Logger LOG = LoggerFactory.getLogger(DataSourceChangeListeners.class);
}
