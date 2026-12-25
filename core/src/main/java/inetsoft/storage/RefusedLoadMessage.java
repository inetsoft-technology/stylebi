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
package inetsoft.storage;

import java.io.Serializable;

/**
 * Cluster message sent when a node did not reload a key-value store from its engine.
 */
public class RefusedLoadMessage implements Serializable {
   public RefusedLoadMessage(String storeId, String node, int mapSize, int missingCount,
                             int engineSize)
   {
      this.storeId = storeId;
      this.node = node;
      this.mapSize = mapSize;
      this.missingCount = missingCount;
      this.engineSize = engineSize;
   }

   public String getStoreId() {
      return storeId;
   }

   public String getNode() {
      return node;
   }

   public int getMapSize() {
      return mapSize;
   }

   public int getMissingCount() {
      return missingCount;
   }

   public int getEngineSize() {
      return engineSize;
   }

   private final String storeId;
   private final String node;
   private final int mapSize;
   private final int missingCount;
   private final int engineSize;
   private static final long serialVersionUID = 1L;
}
