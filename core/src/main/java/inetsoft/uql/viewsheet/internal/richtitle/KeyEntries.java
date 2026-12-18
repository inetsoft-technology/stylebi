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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.util.List;

/**
 * The entries a host records for a key. Implementations define equals over the entries, the
 * total and the gap.
 */
public interface KeyEntries {
   /**
    * @return the recorded entries, at most the host's limit.
    */
   List<KeyEntry> entries();

   /**
    * @return the number of entries the legend has, recorded or not.
    */
   int total();

   /**
    * @return the gap between entries.
    */
   int entryGap();

   KeyEntries NONE = new KeyEntries() {
      @Override
      public List<KeyEntry> entries() {
         return List.of();
      }

      @Override
      public int total() {
         return 0;
      }

      @Override
      public int entryGap() {
         return 0;
      }
   };
}
