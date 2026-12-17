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

import java.awt.Color;
import java.io.Serializable;
import java.util.Objects;

/**
 * An immutable colour of a title run or cell box, a fixed colour or a tone.
 */
public final class RunColor implements Serializable {
   /**
    * Which part of a tone a colour is used for.
    */
   public enum Role {
      INK, FILL
   }

   private RunColor(Color color, Tone tone) {
      this(color, tone, null);
   }

   private RunColor(Color color, Tone tone, SeriesKey series) {
      this.color = color;
      this.tone = tone;
      this.series = series;
   }

   /**
    * @return a colour that follows a series of the chart, or null for a null key.
    */
   public static RunColor series(SeriesKey key) {
      return key == null ? null : new RunColor(null, null, key);
   }

   /**
    * @return the series, or null for a fixed colour or a tone.
    */
   public SeriesKey getSeries() {
      return series;
   }

   public static RunColor fixed(Color color) {
      return color == null ? null : new RunColor(color, null);
   }

   public static RunColor tone(Tone tone) {
      return tone == null ? null : new RunColor(null, tone);
   }

   /**
    * @return the fixed colour, or null for a tone.
    */
   public Color getColor() {
      return color;
   }

   /**
    * @return the tone, or null for a fixed colour.
    */
   public Tone getTone() {
      return tone;
   }

   /**
    * The colour for a role in a look; a fixed colour ignores both.
    */
   public Color resolve(Role role, boolean dark) {
      if(series != null) {
         return null;
      }

      if(tone == null) {
         return color;
      }

      return role == Role.FILL ? tone.fill(dark) : tone.ink(dark);
   }

   /**
    * The colour as {@code #rrggbb}, lower case, or {@code tone:<name>} for a tone.
    */
   public String toAttribute() {
      if(series != null) {
         return SERIES_PREFIX + series.toAttribute();
      }

      if(tone != null) {
         return TONE_PREFIX + tone.getName();
      }

      return String.format("#%06x", color.getRGB() & 0xffffff);
   }

   /**
    * Parses a {@code #rrggbb} or {@code tone:<name>} value.
    * @return the colour, or null for null, empty or unrecognised text.
    */
   public static RunColor parse(String text) {
      if(text == null) {
         return null;
      }

      if(text.startsWith(SERIES_PREFIX)) {
         return series(SeriesKey.parse(text.substring(SERIES_PREFIX.length())));
      }

      if(text.startsWith(TONE_PREFIX)) {
         return tone(Tone.of(text.substring(TONE_PREFIX.length())));
      }

      if(text.length() != 7 || text.charAt(0) != '#') {
         return null;
      }

      try {
         return new RunColor(new Color(Integer.parseInt(text.substring(1), 16)), null);
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof RunColor && Objects.equals(color, ((RunColor) obj).color) &&
         tone == ((RunColor) obj).tone && Objects.equals(series, ((RunColor) obj).series);
   }

   @Override
   public int hashCode() {
      return Objects.hash(color, tone, series);
   }

   @Override
   public String toString() {
      return toAttribute();
   }

   private static final String TONE_PREFIX = "tone:";
   private static final String SERIES_PREFIX = "series:";
   private final Color color;
   private final Tone tone;
   private final SeriesKey series;
}
