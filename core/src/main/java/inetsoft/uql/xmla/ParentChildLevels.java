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
package inetsoft.uql.xmla;

import java.util.*;

/**
 * Places the members of a hierarchy whose Execute answer disagrees with its Discover levels.
 * <p>
 * Some servers (eMondrian) advertise a parent-child hierarchy in Discover as SSAS style levels
 * <code>[H].[Level 01..N]</code>, but return every member of it from Execute with the single
 * real level (<code>LName=[H].[Employee Id]</code>, <code>LNum=1</code>). The level number of
 * the member is then useless for placing it in the column of its Discover level. When the
 * member's level name is not one of the hierarchy's Discover level unique names, the level
 * number and the ancestors are derived from the member unique name path instead.
 * <p>
 * Servers whose Execute answer agrees with Discover (SSAS, classic Mondrian, ordinary
 * hierarchies) are never changed: the level name is found among the Discover levels and
 * {@link #resolve} returns null.
 */
final class ParentChildLevels {
   private ParentChildLevels() {
   }

   /**
    * The placement of one member.
    */
   static final class Resolution {
      Resolution(int levelNumber, Map<Integer, MemberObject> ancestors) {
         this.levelNumber = levelNumber;
         this.ancestors = ancestors;
      }

      /**
       * The Discover level number of the member.
       */
      final int levelNumber;

      /**
       * The ancestors, by their Discover level number (lower than the member's).
       */
      final Map<Integer, MemberObject> ancestors;
   }

   /**
    * Check whether the member needs to be placed by its unique name path and, if so, compute
    * its level number and ancestors.
    *
    * @param mobj   the member just parsed; hierarchy, uName, caption and lName must be set.
    * @param levels the Discover levels of the hierarchy.
    *
    * @return the resolution, or null to keep the level number the server reported.
    */
   static Resolution resolve(MemberObject mobj, List<DimMember> levels) {
      if(mobj == null || mobj.hierarchy == null || mobj.uName == null || mobj.lName == null ||
         levels == null || levels.size() < 2)
      {
         return null;
      }

      // the (All) member is at level 0, nothing to place by path
      if(mobj.lNum <= 0) {
         return null;
      }

      for(DimMember level : levels) {
         if(mobj.lName.equals(level.getUniqueName())) {
            // Execute agrees with Discover
            return null;
         }
      }

      List<String> hier = split(mobj.hierarchy);
      List<String> path = split(mobj.uName);

      // key form unique names (SSAS "&[key]") or anything unparsable keep the reported level
      if(hier == null || path == null || path.size() <= hier.size() ||
         !path.subList(0, hier.size()).equals(hier))
      {
         return null;
      }

      int depth = path.size() - hier.size();
      String last = path.get(path.size() - 1);

      // the data member of a parent, "[H].[Parent].[4]" with the caption of the parent, sits
      // under the parent in the path but is not a member of the next level
      if(mobj.caption != null && !mobj.caption.equals(last) && last.matches("\\d+")) {
         return null;
      }

      // the reported number is already the right one, keep the cached ancestor lookup
      if(depth == mobj.lNum || findLevel(levels, depth) == null) {
         return null;
      }

      Map<Integer, MemberObject> ancestors = new HashMap<>();

      for(int n = 1; n < depth; n++) {
         DimMember level = findLevel(levels, n);

         if(level == null) {
            continue;
         }

         List<String> prefix = path.subList(0, hier.size() + n);
         MemberObject anc = new MemberObject(join(prefix));
         anc.hierarchy = mobj.hierarchy;
         anc.lName = level.getUniqueName();
         anc.lNum = n;
         anc.caption = prefix.get(prefix.size() - 1);
         anc.fullCaption = "[" + anc.caption + "]";
         ancestors.put(n, anc);
      }

      return new Resolution(depth, ancestors);
   }

   private static DimMember findLevel(List<DimMember> levels, int number) {
      for(DimMember level : levels) {
         if(level.getNumber() == number) {
            return level;
         }
      }

      return null;
   }

   /**
    * Split a unique name of the form <code>[a].[b]</code> into its unescaped segments.
    *
    * @return the segments, or null if the name is not made of bracketed segments only.
    */
   static List<String> split(String name) {
      List<String> segs = new ArrayList<>();
      int len = name.length();
      int i = 0;

      while(i < len) {
         if(name.charAt(i) != '[') {
            return null;
         }

         StringBuilder seg = new StringBuilder();
         i++;
         boolean closed = false;

         while(i < len) {
            char c = name.charAt(i);

            if(c == ']') {
               if(i + 1 < len && name.charAt(i + 1) == ']') {
                  seg.append(']');
                  i += 2;
                  continue;
               }

               closed = true;
               i++;
               break;
            }

            seg.append(c);
            i++;
         }

         if(!closed) {
            return null;
         }

         segs.add(seg.toString());

         if(i < len) {
            // next segment must follow a '.' and a '['
            if(name.charAt(i) != '.' || i + 1 >= len || name.charAt(i + 1) != '[') {
               return null;
            }

            i++;
         }
      }

      return segs.isEmpty() ? null : segs;
   }

   private static String join(List<String> segs) {
      StringBuilder buf = new StringBuilder();

      for(String seg : segs) {
         if(buf.length() > 0) {
            buf.append('.');
         }

         buf.append('[').append(seg.replace("]", "]]")).append(']');
      }

      return buf.toString();
   }
}
