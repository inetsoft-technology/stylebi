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
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the Predecessor value of a Gantt row into links.
 * <p>
 * The value is a list separated by <code>,</code> or <code>;</code>. A token is
 * <code>id</code>, <code>idTYPE</code>, <code>idTYPE+n</code> or <code>idTYPE-n</code>
 * (TYPE is FS, SS, FF or SF, case-insensitive; n is a number of days). A token that exactly
 * equals a known task id is that id. A bound type and lag fill in whatever a token does not
 * give itself. A token without a type code is simply an id, even if it contains a sign and
 * digits (<code>PROJ-12</code>). A token that is only a type code (<code>SS</code>) or only a
 * signed number (<code>+2</code>) is malformed and skipped, unless it is a known id.
 */
public final class GanttLinkParser {
   private GanttLinkParser() {
   }

   /**
    * Gets the text a task id is matched by: trimmed text, and an integral number as its
    * integral text (<code>1</code>, <code>1.0</code> and <code>"1"</code> all give "1").
    *
    * @return the key, or null for null or blank.
    */
   public static String idKey(Object value) {
      if(value == null) {
         return null;
      }

      String text;

      if(value instanceof Number) {
         double d = ((Number) value).doubleValue();

         if(!Double.isNaN(d) && !Double.isInfinite(d) && d == Math.rint(d) &&
            Math.abs(d) < 1e15)
         {
            text = Long.toString((long) d);
         }
         else {
            text = value.toString().trim();
         }
      }
      else {
         text = value.toString().trim();
      }

      return text.isEmpty() ? null : text;
   }

   /**
    * Parses the links that end at a successor task.
    *
    * @param successorId      the id of the row's task.
    * @param predecessorValue the Predecessor cell (text or number), may be null.
    * @param typeValue        the bound Link Type cell, may be null.
    * @param lagValue         the bound Lag cell (number or text), may be null.
    * @param knownIds         the ids of all tasks (as {@link #idKey}), or null if not known.
    *                         It only decides how an ambiguous token is read; ids that are
    *                         not in it are still returned.
    * @return the links in token order, never null.
    */
   public static List<GanttLink> parse(Object successorId, Object predecessorValue,
                                       Object typeValue, Object lagValue, Set<String> knownIds)
   {
      List<GanttLink> list = new ArrayList<>();
      String successor = idKey(successorId);

      if(successor == null || predecessorValue == null) {
         return list;
      }

      GanttLinkType boundType = GanttLinkType.of(
         typeValue == null ? null : typeValue.toString(), GanttLinkType.FS);
      double boundLag = toLag(lagValue);
      String text = predecessorValue instanceof Number ?
         idKey(predecessorValue) : predecessorValue.toString();

      if(text == null) {
         return list;
      }

      for(String part : text.split("[,;]")) {
         String token = part.trim();

         if(token.isEmpty()) {
            continue;
         }

         if(knownIds != null && knownIds.contains(token)) {
            list.add(new GanttLink(token, successor, boundType, boundLag));
            continue;
         }

         Matcher m = TOKEN.matcher(token);

         if(m.matches()) {
            GanttLinkType type = GanttLinkType.of(m.group(2), boundType);
            double lag = m.group(3) == null ? boundLag : toLag(m.group(3));
            list.add(new GanttLink(m.group(1), successor, type, lag));
         }
         else if(!MALFORMED.matcher(token).matches()) {
            list.add(new GanttLink(token, successor, boundType, boundLag));
         }
      }

      return list;
   }

   /**
    * Packs links back into a Predecessor value: <code>T02,T03,T04SS+2</code>. The type is
    * written when it is not FS or when there is a lag, the lag when it is not zero (rounded
    * to whole days, with a sign).
    */
   public static String pack(List<GanttLink> links) {
      StringBuilder sb = new StringBuilder();

      for(GanttLink link : links) {
         long lag = Math.round(link.lag());

         if(sb.length() > 0) {
            sb.append(',');
         }

         sb.append(link.predecessor());

         if(link.type() != GanttLinkType.FS || lag != 0) {
            sb.append(link.type().name());
         }

         if(lag != 0) {
            sb.append(lag > 0 ? "+" : "").append(lag);
         }
      }

      return sb.toString();
   }

   private static double toLag(Object value) {
      double lag = 0;

      if(value instanceof Number) {
         lag = ((Number) value).doubleValue();
      }
      else if(value != null) {
         try {
            lag = Double.parseDouble(value.toString().trim());
         }
         catch(NumberFormatException ex) {
            // non-numeric lag is 0
         }
      }

      return Double.isNaN(lag) || Double.isInfinite(lag) ? 0 : lag;
   }

   private static final Pattern TOKEN = Pattern.compile(
      "(.+?)(FS|SS|FF|SF)([+-]\\d+(?:\\.\\d+)?)?", Pattern.CASE_INSENSITIVE);
   // a bare type code (optionally with a lag), or a sign and digits only
   private static final Pattern MALFORMED = Pattern.compile(
      "(?:FS|SS|FF|SF)(?:[+-]\\d+(?:\\.\\d+)?)?|[+-]\\d+(?:\\.\\d+)?", Pattern.CASE_INSENSITIVE);
}
