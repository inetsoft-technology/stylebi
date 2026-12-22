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

import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.Serializable;
import java.util.Objects;

/**
 * A font or character problem found in one rich title run.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class RichTitleFinding implements Serializable {
   public enum Kind { FONT, GLYPH, SCRIPT, COMPARISON }

   public enum Field {
      FONT, VALUE, NULL_TEXT, STATE_WORD, TOOLTIP, DRIVER, LEADING_DRIVER, RULE, TARGET
   }

   private RichTitleFinding(Kind kind, Field field, String rule, String family, String chars,
                            String message)
   {
      this.kind = kind;
      this.field = field;
      this.rule = rule;
      this.family = family;
      this.chars = chars;
      this.message = message;
   }

   /**
    * @return a finding for a font the server lacks.
    */
   public static RichTitleFinding font(Field field, String rule, String family) {
      return new RichTitleFinding(Kind.FONT, field, rule, family, null, null);
   }

   /**
    * @return a finding for characters the font can't draw.
    */
   public static RichTitleFinding glyph(Field field, String rule, String family, String chars) {
      return new RichTitleFinding(Kind.GLYPH, field, rule, family, chars, null);
   }

   /**
    * @return a finding for an expression that failed.
    */
   public static RichTitleFinding script(Field field, String message) {
      return new RichTitleFinding(Kind.SCRIPT, field, null, null, null, message);
   }

   /**
    * @return a finding for an expression that reads a date comparison the chart doesn't have.
    */
   public static RichTitleFinding comparison(Field field, String message) {
      return new RichTitleFinding(Kind.COMPARISON, field, null, null, null, message);
   }

   public Kind getKind() {
      return kind;
   }

   public Field getField() {
      return field;
   }

   public String getRule() {
      return rule;
   }

   public String getFamily() {
      return family;
   }

   public String getChars() {
      return chars;
   }

   public String getMessage() {
      return message;
   }

   @Override
   public boolean equals(Object obj) {
      if(this == obj) {
         return true;
      }

      if(!(obj instanceof RichTitleFinding)) {
         return false;
      }

      RichTitleFinding that = (RichTitleFinding) obj;
      return kind == that.kind && field == that.field && Objects.equals(rule, that.rule) &&
         Objects.equals(family, that.family) && Objects.equals(chars, that.chars) &&
         Objects.equals(message, that.message);
   }

   @Override
   public int hashCode() {
      return Objects.hash(kind, field, rule, family, chars, message);
   }

   @Override
   public String toString() {
      return "RichTitleFinding[" + kind + ", " + field + ", " + rule + ", " + family + ", " +
         chars + ", " + message + "]";
   }

   private final Kind kind;
   private final Field field;
   private final String rule;
   private final String family;
   private final String chars;
   private final String message;
}
