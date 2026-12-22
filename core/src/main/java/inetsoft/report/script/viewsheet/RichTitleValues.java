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
package inetsoft.report.script.viewsheet;

import inetsoft.report.StyleFont;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;

import java.awt.Color;
import java.awt.Font;
import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.text.Format;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts between the values of a rich title's script properties and its model.
 */
final class RichTitleValues {
   private RichTitleValues() {
   }

   /**
    * The result for a value the property doesn't take.
    */
   static final Object INVALID = new Object();

   /**
    * @param series true if a colour may follow a series.
    * @return the value as the model keeps it, null for null, or INVALID; it never fails.
    */
   static Object toModel(TitleProperty prop, Object value, boolean series, RichTitleHost host) {
      if(value == null) {
         return null;
      }

      switch(prop) {
      case VALUE:
      case DRIVER:
      case TARGET:
         return scalar(value);
      case VISIBLE:
      case SHOW_STATE_WORD:
         return orInvalid(bool(value));
      case COLOR:
      case TRACK:
      case BACKGROUND:
      case FOREGROUND:
         return orInvalid(color(value, series, host));
      case FONT:
         return orInvalid(font(value));
      case FORMAT:
         return orInvalid(format(value));
      case NULL_TEXT:
      case TOOLTIP:
      case ALT_TEXT:
         return textOrInvalid(value);
      case SHAPE:
         return orInvalid(value instanceof CharSequence ?
            SymbolShape.of(value.toString().trim(), null) : null);
      case POLARITY:
         return polarity(value);
      case MAX_LINES:
         Integer lines = integer(value);
         return lines != null && (lines == 1 || lines == 2) ? lines : INVALID;
      default:
         return INVALID;
      }
   }

   private static Object orInvalid(Object value) {
      return value == null ? INVALID : value;
   }

   // a number, text, boolean or date; the first item of an array, as for a variable
   private static Object scalar(Object value) {
      while(value != null && value.getClass().isArray()) {
         value = Array.getLength(value) == 0 ? null : Array.get(value, 0);
      }

      if(value instanceof CharSequence || value instanceof Character) {
         return value.toString();
      }

      if(TitleRun.isEmptyValue(value)) {
         return null;
      }

      return value instanceof Number || value instanceof Boolean || value instanceof Date ?
         value : INVALID;
   }

   // a number that is NaN or infinite is null, as everywhere in scripts
   static Object textOrInvalid(Object value) {
      if(TitleRun.isEmptyValue(value)) {
         return null;
      }

      return value instanceof CharSequence || value instanceof Number ? text(value) : INVALID;
   }

   /**
    * @return a string, or a number as a script writes it: 5 for 5.0.
    */
   static String text(Object value) {
      if(value instanceof Double || value instanceof Float) {
         double number = ((Number) value).doubleValue();
         return Double.isNaN(number) || Double.isInfinite(number) ? String.valueOf(number) :
            plain(new BigDecimal(value.toString()));
      }

      return value instanceof BigDecimal ? plain((BigDecimal) value) : String.valueOf(value);
   }

   private static String plain(BigDecimal number) {
      // no double has an exponent like that, and its zeros could fill the memory
      if(Math.abs((long) number.scale()) > MAX_SCALE) {
         return number.toString();
      }

      return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
   }

   private static Boolean bool(Object value) {
      if(value instanceof Boolean) {
         return (Boolean) value;
      }

      if(value instanceof Number) {
         double number = ((Number) value).doubleValue();
         return number == 1 ? Boolean.TRUE : number == 0 ? Boolean.FALSE : null;
      }

      String text = value instanceof CharSequence ? value.toString().trim() : "";
      return "true".equalsIgnoreCase(text) ? Boolean.TRUE :
         "false".equalsIgnoreCase(text) ? Boolean.FALSE : null;
   }

   /**
    * @return a whole number or the text of one, or null for anything else.
    */
   static Integer integer(Object value) {
      if(value instanceof Number) {
         double number = ((Number) value).doubleValue();
         return number == (int) number ? (int) number : null;
      }

      if(!(value instanceof CharSequence)) {
         return null;
      }

      Matcher matcher = INTEGER.matcher(value.toString().trim());
      return matcher.matches() ? Integer.valueOf(matcher.group(1)) : null;
   }

   private static Object polarity(Object value) {
      String text = value instanceof CharSequence ? value.toString().trim() : null;
      return "none".equalsIgnoreCase(text) ? RichTitle.NO_POLARITY : orInvalid(Polarity.of(text));
   }

   // #rrggbb, a tone's name, series:<name>, their stored forms, or a colour object
   private static RunColor color(Object value, boolean series, RichTitleHost host) {
      if(value instanceof Color) {
         return RunColor.fixed(new Color(((Color) value).getRGB() & 0xffffff));
      }

      if(!(value instanceof CharSequence)) {
         return null;
      }

      String text = value.toString().trim();

      if(HEX.matcher(text).matches()) {
         return RunColor.parse(text);
      }

      if(startsWith(text, SERIES)) {
         return series ? host.seriesColor(text.substring(SERIES.length())) : null;
      }

      String tone = startsWith(text, TONE) ? text.substring(TONE.length()) : text;
      return RunColor.tone(Tone.of(tone.toLowerCase(Locale.ROOT)));
   }

   private static boolean startsWith(String text, String prefix) {
      return text.regionMatches(true, 0, prefix, 0, prefix.length());
   }

   /**
    * @return the colour as a script can write it back, or null for none.
    */
   static String colorText(RunColor color, RichTitleHost host) {
      if(color == null) {
         return null;
      }

      if(color.getTone() != null) {
         return color.getTone().getName();
      }

      String name = color.getSeries() == null ? null : host.seriesName(color.getSeries());
      return name == null ? color.toAttribute() : SERIES + name;
   }

   // a font object or family-STYLE-size
   private static Font font(Object value) {
      if(value instanceof Font) {
         return (Font) value;
      }

      String text = value instanceof CharSequence ? value.toString().trim() : "";
      Matcher matcher = FONT.matcher(text);

      // the pattern recurses per style word
      if(text.length() > MAX_FONT_LENGTH || !matcher.matches() ||
         Integer.parseInt(matcher.group(3)) == 0)
      {
         return null;
      }

      // a dash inside a family is written as a slash
      return StyleFont.decode(matcher.group(1).replace('-', '/') + "-" +
                              matcher.group(2).toUpperCase(Locale.ROOT) + "-" + matcher.group(3));
   }

   /**
    * @return the name and the pattern of a format, or null for none.
    */
   static String[] formatParts(XFormatInfo format) {
      return format == null || format.getFormat() == null ? null :
         new String[] { format.getFormat(), format.getFormatSpec() };
   }

   // [name, pattern], a name, a number pattern with # or 0, or a date pattern
   private static XFormatInfo format(Object value) {
      String name;
      String spec = null;

      if(value instanceof Object[] parts) {
         if(parts.length == 0 || parts.length > 2 || !(parts[0] instanceof CharSequence) ||
            parts.length == 2 && parts[1] != null && !(parts[1] instanceof CharSequence))
         {
            return null;
         }

         name = parts[0].toString().trim();
         spec = parts.length < 2 || parts[1] == null ? null : parts[1].toString();
      }
      else if(value instanceof CharSequence) {
         name = value.toString().trim();

         if(!FORMATS.contains(name)) {
            spec = value.toString();
            name = spec.indexOf('#') >= 0 || spec.indexOf('0') >= 0 ?
               TableFormat.DECIMAL_FORMAT : TableFormat.DATE_FORMAT;
         }
      }
      else {
         return null;
      }

      return isFormat(name, spec) ? new XFormatInfo(name, spec) : null;
   }

   // tried here, since the title's format lookup shows the viewer a message for a bad pattern
   private static boolean isFormat(String name, String spec) {
      if(!FORMATS.contains(name)) {
         return false;
      }

      if(spec == null) {
         return !TableFormat.MESSAGE_FORMAT.equals(name);
      }

      try {
         Format format;
         Object sample = 1234.5;

         switch(name) {
         case TableFormat.DECIMAL_FORMAT:
            format = new ExtendedDecimalFormat(spec);
            break;
         case TableFormat.MESSAGE_FORMAT:
            format = new MessageFormat(Tool.decodeNL(spec));
            sample = new Object[] { sample };
            break;
         case TableFormat.DATE_FORMAT:
         case TableFormat.TIME_FORMAT:
         case TableFormat.TIMEINSTANT_FORMAT:
            format = spec.isBlank() ? null : Tool.createDateFormat(spec, Locale.getDefault());
            sample = new Date(0);
            break;
         case TableFormat.DURATION_FORMAT:
         case TableFormat.DURATION_FORMAT_PAD_NON:
            format = new DurationFormat(spec);
            break;
         default:
            // the other formats have no pattern
            return true;
         }

         return format != null && format.format(sample) != null;
      }
      catch(RuntimeException ex) {
         return false;
      }
   }

   /**
    * @return a value for a log line, cut when long.
    */
   static String describe(Object value) {
      if(value instanceof CharSequence) {
         String text = value.toString().replaceAll("\\s+", " ");
         return "\"" + (text.length() > 60 ? text.substring(0, 60) + "..." : text) + "\"";
      }

      if(value instanceof Number) {
         return text(value);
      }

      if(value == null || value instanceof Boolean || value instanceof Color ||
         value instanceof Font || value instanceof Date)
      {
         return String.valueOf(value);
      }

      return value.getClass().isArray() ? "[array]" : "[object]";
   }

   private static final int MAX_SCALE = 1100;
   private static final int MAX_FONT_LENGTH = 200;
   private static final String SERIES = "series:";
   private static final String TONE = "tone:";
   private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");
   private static final Pattern INTEGER = Pattern.compile("([+-]?\\d{1,9})(?:\\.0*)?");
   private static final Pattern FONT = Pattern.compile(
      "(.*\\S)-((?:PLAIN|BOLD|ITALIC|UNDERLINE|STRIKETHROUGH|SUPERSCRIPT|SUBSCRIPT|SHADOW|" +
      "SMALLCAPS|ALLCAPS)+)-(\\d{1,3})", Pattern.CASE_INSENSITIVE);
   private static final Set<String> FORMATS = Set.of(
      TableFormat.DATE_FORMAT, TableFormat.TIME_FORMAT, TableFormat.TIMEINSTANT_FORMAT,
      TableFormat.DECIMAL_FORMAT, TableFormat.CURRENCY_FORMAT, TableFormat.PERCENT_FORMAT,
      TableFormat.MESSAGE_FORMAT, TableFormat.DURATION_FORMAT,
      TableFormat.DURATION_FORMAT_PAD_NON);
}
