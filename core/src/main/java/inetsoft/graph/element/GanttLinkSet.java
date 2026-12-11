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
package inetsoft.graph.element;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * An insertion ordered set of links. Self links and a repeat of (predecessor, successor,
 * type) are ignored, the first one wins.
 */
public final class GanttLinkSet {
   /**
    * Adds a link.
    *
    * @return true if the link was added, false if it was a self link or a repeat.
    */
   public boolean add(GanttLink link) {
      if(link.predecessor().equals(link.successor())) {
         return false;
      }

      if(!keys.add(link.predecessor() + '\u0000' + link.successor() + '\u0000' + link.type())) {
         return false;
      }

      links.add(link);
      return true;
   }

   /**
    * Gets the links in the order they were added.
    */
   public List<GanttLink> links() {
      return List.copyOf(links);
   }

   private final Set<String> keys = new LinkedHashSet<>();
   private final List<GanttLink> links = new ArrayList<>();
}
