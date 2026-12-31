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

import inetsoft.uql.XFormatInfo;

import java.io.Serializable;
import java.util.*;

/**
 * The points a host gives its title's trends: one value per period, oldest first, evenly
 * spaced.
 * @param values the values; null is a gap, and so are NaN and infinite ones.
 * @param format the format the values are spoken in, or null for the title's.
 */
public record TrendPoints(List<Double> values, XFormatInfo format) implements Serializable {
   /**
    * No points.
    */
   public static final TrendPoints NONE = new TrendPoints(List.of(), null);

   public TrendPoints {
      List<Double> copy = new ArrayList<>();

      if(values != null) {
         for(Double value : values) {
            copy.add(value == null || !Double.isFinite(value) ? null : value);
         }
      }

      values = Collections.unmodifiableList(copy);
      format = format == null ? null : (XFormatInfo) format.clone();
   }

   /**
    * @return true if at least two values are not gaps.
    */
   public boolean isDrawable() {
      return values.stream().filter(Objects::nonNull).limit(2).count() == 2;
   }

   /**
    * @return the oldest value that is not a gap, or null for none.
    */
   public Double first() {
      return values.stream().filter(Objects::nonNull).findFirst().orElse(null);
   }

   /**
    * @return the newest value that is not a gap, or null for none.
    */
   public Double last() {
      for(int i = values.size() - 1; i >= 0; i--) {
         if(values.get(i) != null) {
            return values.get(i);
         }
      }

      return null;
   }
}
