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

import inetsoft.sree.internal.cluster.SingletonCallableTask;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code ExportKeysTask} is a cluster singleton task that lists the keys of a key-value or blob
 * store, with the size of the blob data each key references, so that the store can be exported
 * in batches by {@link ExportStorageTask}. It reads no values and no blob data, so it holds the
 * singleton thread only for as long as it takes to walk the keys.
 */
public class ExportKeysTask implements SingletonCallableTask<ExportKeysTask.Keys> {
   /**
    * Creates a new instance of {@code ExportKeysTask}.
    *
    * @param id the unique identifier of the store.
    */
   public ExportKeysTask(String id) {
      this.id = id;
   }

   @Override
   public Keys call() throws Exception {
      // Do not back up the plugins, initialization will install/upgrade plugins
      if(id.equals("plugins")) {
         return new Keys(new String[0], new long[0]);
      }

      List<String> keys = new ArrayList<>();
      List<Long> sizes = new ArrayList<>();

      KeyValueTask.getServiceBean(KeyValueEngine.class).<Object>stream(id).forEach(pair -> {
         keys.add(pair.getKey());
         sizes.add(pair.getValue() instanceof Blob ? ((Blob<?>) pair.getValue()).getLength() : 0L);
      });

      return new Keys(keys.toArray(new String[0]), sizes.stream().mapToLong(Long::longValue).toArray());
   }

   private final String id;

   /**
    * The keys of a store and the length of the blob data of each key, in the order of the store.
    */
   public static final class Keys implements Serializable {
      Keys(String[] keys, long[] sizes) {
         this.keys = keys;
         this.sizes = sizes;
      }

      public String[] getKeys() {
         return keys;
      }

      public long[] getSizes() {
         return sizes;
      }

      private final String[] keys;
      private final long[] sizes;
   }
}
