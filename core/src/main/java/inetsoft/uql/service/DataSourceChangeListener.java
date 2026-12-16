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

/**
 * A neutral extension point notified after a data source has been saved, removed or renamed in
 * the {@link DataSourceRegistry}, or after its meta data has been refreshed. A listener is
 * registered with {@link DataSourceChangeListeners}.
 *
 * <p>A notification is made on the node that performed the change only, on the thread of the
 * writer and while the registry lock is held. An implementation must return quickly (hand the
 * work to another thread) and must not call back into the registry. A listener that throws never
 * fails or rolls back the change.</p>
 */
public interface DataSourceChangeListener {
   /**
    * Called after a data source was created or edited.
    *
    * @param orgId  the id of the organization the change was made in.
    * @param before the data source before the edit as read from the registry, or {@code null} if
    *               the data source was created (or could not be read). Where the caller edited
    *               the stored instance in place it can equal {@code after}.
    * @param after  the saved data source.
    */
   default void onSaved(String orgId, XDataSource before, XDataSource after) {
   }

   /**
    * Called after a data source was removed.
    *
    * @param orgId   the id of the organization the change was made in.
    * @param removed the removed data source, or {@code null} if it could not be read.
    * @param path    the path the data source had.
    */
   default void onRemoved(String orgId, XDataSource removed, String path) {
   }

   /**
    * Called after a data source was renamed or moved. The id of the data source is kept.
    *
    * @param orgId   the id of the organization the change was made in.
    * @param ds      the data source, under its new name.
    * @param oldPath the path before.
    * @param newPath the path after.
    */
   default void onRenamed(String orgId, XDataSource ds, String oldPath, String newPath) {
   }

   /**
    * Called after the cached meta data of a data source was refreshed.
    *
    * @param orgId  the id of the organization of the current thread.
    * @param dxName the name of the data source, or {@code null} if the meta data of all data
    *               sources was refreshed.
    */
   default void onMetadataRefreshed(String orgId, String dxName) {
   }
}
