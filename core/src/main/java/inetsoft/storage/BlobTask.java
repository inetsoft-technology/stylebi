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
package inetsoft.storage;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedLong;

import org.slf4j.LoggerFactory;

import java.io.FileNotFoundException;
import java.io.Serializable;
import java.util.Map;
import java.util.Set;

/**
 * {@code BlobTask} is a specialization of {@link KeyValueTask} that performs operations on the
 * key-value store that backs a blob store.
 *
 * @param <T>
 */
public abstract class BlobTask<T extends Serializable> extends KeyValueTask<Blob<T>> {
   /**
    * Creates a new instance of {@code BlobTask}.
    *
    * @param id the unique identifier of the blob store.
    */
   public BlobTask(String id) {
      super(id);
   }

   /**
    * Creates the exception for a blob that the key-value engine of this node does not have. When
    * the distributed map still has an entry for the path, the engine is not the one that backs the
    * map, so the message says so and the situation is logged.
    *
    * @param path      the path of the blob.
    * @param operation the failed operation, such as "rename".
    *
    * @return the exception to throw.
    */
   protected FileNotFoundException blobMissing(String path, String operation) {
      if(!getMap().containsKey(path)) {
         return new FileNotFoundException(path);
      }

      String message = path + ": cannot " + operation + " the blob, it is in the distributed map " +
         "of blob store '" + getId() + "' but not in the key-value engine of this node, which " +
         "may not be this cluster's repository";
      LoggerFactory.getLogger(getClass()).warn(message);
      return new FileNotFoundException(message);
   }

   /**
    * Gets the map that contains the references to the file digests.
    *
    * @return the reference map.
    */
   protected Map<String, Set<String>> getReferenceMap() {
      Cluster cluster = getCluster();
      return cluster.getReplicatedMap("inetsoft.storage.kv." + getId() + "Refs");
   }

   /**
    * Gets the distributed long that contains the cached last modified time of the blob store.
    *
    * @return the last modified timestamp.
    */
   protected DistributedLong getLastModified() {
      Cluster cluster = getCluster();
      return cluster.getLong("inetsoft.storage.blob.ts." + getId());
   }
}
