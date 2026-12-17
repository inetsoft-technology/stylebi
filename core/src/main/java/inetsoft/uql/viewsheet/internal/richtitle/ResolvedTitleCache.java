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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.awt.Insets;
import java.util.*;
import java.util.function.Supplier;

/**
 * Keeps the few most recently resolved titles, so repeated lookups at the same width and
 * with the same content do not lay the title out again.
 */
public final class ResolvedTitleCache {
   /**
    * Gets the kept title for an equal key, or resolves and keeps one.
    * @param lead the width the rows beside the lane's top right keep clear, 0 for none.
    * @param resolve lays the title out on a miss.
    */
   public synchronized ResolvedRichTitle get(RichTitle rt, Map<String, RunContent> content,
                                             Insets insets, int laneWidth, int minLaneHeight,
                                             int authorHeight, boolean dark, int lead,
                                             Supplier<ResolvedRichTitle> resolve)
   {
      Key probe = new Key(rt, content, insets, laneWidth, minLaneHeight, authorHeight, dark,
                          lead);
      ResolvedRichTitle kept = entries.get(probe);

      if(kept != null) {
         return kept;
      }

      ResolvedRichTitle result = resolve.get();
      entries.put(new Key(rt.clone(), new HashMap<>(content),
                          insets == null ? null : (Insets) insets.clone(), laneWidth,
                          minLaneHeight, authorHeight, dark, lead),
                  result);
      return result;
   }

   private static final int CAPACITY = 4;

   private final Map<Key, ResolvedRichTitle> entries =
      new LinkedHashMap<>(CAPACITY + 1, 0.75f, true)
      {
         @Override
         protected boolean removeEldestEntry(Map.Entry<Key, ResolvedRichTitle> eldest) {
            return size() > CAPACITY;
         }
      };

   private record Key(RichTitle rt, Map<String, RunContent> content, Insets insets,
                       int laneWidth, int minLaneHeight, int authorHeight, boolean dark,
                       int lead)
   {
   }
}
