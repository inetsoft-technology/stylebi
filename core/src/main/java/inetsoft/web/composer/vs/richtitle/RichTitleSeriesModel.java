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
package inetsoft.web.composer.vs.richtitle;

import java.io.Serializable;

/**
 * A colour series of the chart, as the dialog lists it.
 */
public class RichTitleSeriesModel implements Serializable {
   /**
    * @return the series key as written after {@code series:}.
    */
   public String getKey() {
      return key;
   }

   public void setKey(String key) {
      this.key = key;
   }

   /**
    * @return the series' text in the legend.
    */
   public String getLabel() {
      return label;
   }

   public void setLabel(String label) {
      this.label = label;
   }

   /**
    * @return the series' colour in the plot as {@code #rrggbb}, or null for none.
    */
   public String getColor() {
      return color;
   }

   public void setColor(String color) {
      this.color = color;
   }

   /**
    * @return true when the colour is assigned to the series rather than taken from the
    *         palette by position.
    */
   public boolean isFixed() {
      return fixed;
   }

   public void setFixed(boolean fixed) {
      this.fixed = fixed;
   }

   /**
    * @return true for a measure, false for a value of a field.
    */
   public boolean isMeasure() {
      return measure;
   }

   public void setMeasure(boolean measure) {
      this.measure = measure;
   }

   /**
    * @return the field of a value, or null for a measure.
    */
   public String getField() {
      return field;
   }

   public void setField(String field) {
      this.field = field;
   }

   /**
    * @return the measure a value belongs to on a multi-style chart, or null.
    */
   public String getAggregate() {
      return aggregate;
   }

   public void setAggregate(String aggregate) {
      this.aggregate = aggregate;
   }

   private String key;
   private String label;
   private String color;
   private boolean fixed;
   private boolean measure;
   private String field;
   private String aggregate;
}
