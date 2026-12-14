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

import inetsoft.util.Tool;

import java.io.Serializable;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Names a series of a chart: a measure, or a value of a field, optionally within a measure.
 */
public final class SeriesKey implements Serializable {
   private SeriesKey(String aggregate, String field, String value) {
      this.aggregate = aggregate;
      this.field = field;
      this.value = value;
   }

   /**
    * @return the key of a measure, or null for a null or empty aggregate.
    */
   public static SeriesKey measure(String aggregate) {
      return aggregate == null || aggregate.isEmpty() ? null :
         new SeriesKey(aggregate, null, null);
   }

   /**
    * @return the key of a value of a field, or null for a null or empty field or a null value.
    */
   public static SeriesKey value(String field, String value) {
      return value(null, field, value);
   }

   /**
    * @return the key of a value of a field within a measure, or null for a null or empty field
    * or a null value.
    */
   public static SeriesKey value(String aggregate, String field, String value) {
      if(field == null || field.isEmpty() || value == null) {
         return null;
      }

      return new SeriesKey(aggregate == null || aggregate.isEmpty() ? null : aggregate, field,
                           value);
   }

   /**
    * @return the measure, or null when the key has none.
    */
   public String getAggregate() {
      return aggregate;
   }

   /**
    * @return the field, or null for a measure key.
    */
   public String getField() {
      return field;
   }

   /**
    * @return the value, or null for a measure key.
    */
   public String getValue() {
      return value;
   }

   public boolean isMeasure() {
      return field == null;
   }

   /**
    * @return a data value as the text a key stores, null for null.
    */
   public static String text(Object dataValue) {
      return dataValue == null ? null : Tool.getDataString(dataValue);
   }

   /**
    * The key as written after {@code series:}: {@code m=<A>}, {@code f=<F>;v=<V>} or
    * {@code f=<F>;v=<V>;m=<A>}, each part URL encoded.
    */
   public String toAttribute() {
      if(isMeasure()) {
         return "m=" + encode(aggregate);
      }

      String text = "f=" + encode(field) + ";v=" + encode(value);
      return aggregate == null ? text : text + ";m=" + encode(aggregate);
   }

   /**
    * @return the key of the text, or null when it is malformed.
    */
   public static SeriesKey parse(String text) {
      if(text == null || text.isEmpty()) {
         return null;
      }

      String m = null;
      String f = null;
      String v = null;

      try {
         for(String part : text.split(";", -1)) {
            int eq = part.indexOf('=');

            if(eq < 0) {
               return null;
            }

            String name = part.substring(0, eq);
            String decoded = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);

            switch(name) {
            case "m":
               m = decoded;
               break;
            case "f":
               f = decoded;
               break;
            case "v":
               v = decoded;
               break;
            default:
               return null;
            }
         }
      }
      catch(IllegalArgumentException ex) {
         return null;
      }

      if(f != null) {
         return value(m, f, v);
      }

      return v == null ? measure(m) : null;
   }

   /**
    * @return the key with a renamed column in its measure and field, or this key when neither
    * uses the column. The value is never changed.
    */
   public SeriesKey renameColumn(String oldName, String newName) {
      String naggregate = renameColumn(aggregate, oldName, newName);
      String nfield = renameColumn(field, oldName, newName);

      if(Objects.equals(naggregate, aggregate) && Objects.equals(nfield, field)) {
         return this;
      }

      return new SeriesKey(naggregate, nfield, value);
   }

   // swaps the column among the arguments of a wrapped name such as First(Sales, OrderDate),
   // keeping any prefix and the formula name, or in a bare name
   private static String renameColumn(String name, String oldName, String newName) {
      if(name == null) {
         return null;
      }

      if(name.equals(oldName)) {
         return newName;
      }

      int open = name.indexOf('(');
      int close = name.lastIndexOf(')');

      if(open <= 0 || close != name.length() - 1 || close < open) {
         return name;
      }

      String[] args = name.substring(open + 1, close).split(", ", -1);

      for(int i = 0; i < args.length; i++) {
         if(args[i].equals(oldName)) {
            args[i] = newName;
         }
      }

      return name.substring(0, open + 1) + String.join(", ", args) + ")";
   }

   private static String encode(String text) {
      return URLEncoder.encode(text, StandardCharsets.UTF_8);
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof SeriesKey)) {
         return false;
      }

      SeriesKey key = (SeriesKey) obj;
      return Objects.equals(aggregate, key.aggregate) && Objects.equals(field, key.field) &&
         Objects.equals(value, key.value);
   }

   @Override
   public int hashCode() {
      return Objects.hash(aggregate, field, value);
   }

   @Override
   public String toString() {
      return toAttribute();
   }

   private final String aggregate;
   private final String field;
   private final String value;
}
