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

import java.util.Comparator;

/**
 * A script that may write to rich titles.
 * @param name the absolute name of the assembly, or of the embedded viewsheet, that has the
 *             script; null for the outermost viewsheet.
 */
public record TitleWriter(Kind kind, String name) implements Comparable<TitleWriter> {
   /**
    * The kinds of scripts, from the weakest to the strongest.
    */
   public enum Kind {
      ON_INIT, ON_LOAD, ASSEMBLY
   }

   /**
    * @return the writer after the assembly, or the viewsheet it is in, was renamed.
    */
   TitleWriter renamed(String oname, String nname) {
      if(name == null || !name.equals(oname) && !name.startsWith(oname + ".")) {
         return this;
      }

      return new TitleWriter(kind, nname + name.substring(oname.length()));
   }

   /**
    * Orders by the kind, then by the name, the stronger last.
    */
   @Override
   public int compareTo(TitleWriter other) {
      return ORDER.compare(this, other);
   }

   private static final Comparator<TitleWriter> ORDER = Comparator.comparing(TitleWriter::kind)
      .thenComparing(TitleWriter::name, Comparator.nullsFirst(Comparator.naturalOrder()));
}
