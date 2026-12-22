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
import java.util.ArrayList;
import java.util.List;

/**
 * What the dialog's comparison menu offers for a chart, with the values its runs get.
 */
public class RichTitleComparisonModel implements Serializable {
   /** The chart has no date comparison, or it's switched off. */
   public static final String NONE = "none";
   /** The settings are incomplete, or the chart they are shared from is gone. */
   public static final String INVALID = "invalid";
   /** The chart's type or binding doesn't suit date comparison. */
   public static final String NOT_APPLIED = "notApplied";

   public RichTitleComparisonModel() {
   }

   /**
    * @return true if date comparison is applied to the chart.
    */
   public boolean isAvailable() {
      return available;
   }

   public void setAvailable(boolean available) {
      this.available = available;
   }

   /**
    * @return why date comparison isn't applied: one of the constants, or null.
    */
   public String getReason() {
      return reason;
   }

   public void setReason(String reason) {
      this.reason = reason;
   }

   /**
    * @return the run value of the comparison label.
    */
   public String getLabelValue() {
      return labelValue;
   }

   public void setLabelValue(String labelValue) {
      this.labelValue = labelValue;
   }

   /**
    * @return the measures a badge can compare, empty for none.
    */
   public List<RichTitleComparisonMeasure> getMeasures() {
      return measures;
   }

   public void setMeasures(List<RichTitleComparisonMeasure> measures) {
      this.measures = measures;
   }

   private boolean available;
   private String reason;
   private String labelValue;
   private List<RichTitleComparisonMeasure> measures = new ArrayList<>();
}
