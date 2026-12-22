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

import inetsoft.web.adhoc.model.FormatInfoModel;

import java.io.Serializable;

/**
 * A measure the dialog's comparison badges can compare.
 */
public class RichTitleComparisonMeasure implements Serializable {
   public RichTitleComparisonMeasure() {
   }

   /**
    * @return the full name as authored.
    */
   public String getName() {
      return name;
   }

   public void setName(String name) {
      this.name = name;
   }

   /**
    * @return the display name.
    */
   public String getLabel() {
      return label;
   }

   public void setLabel(String label) {
      this.label = label;
   }

   /**
    * @return the run value of the change badge.
    */
   public String getChangeValue() {
      return changeValue;
   }

   public void setChangeValue(String changeValue) {
      this.changeValue = changeValue;
   }

   /**
    * @return the run value of the percent change badge.
    */
   public String getPercentValue() {
      return percentValue;
   }

   public void setPercentValue(String percentValue) {
      this.percentValue = percentValue;
   }

   /**
    * @return the measure's own number format, or the default one, never null.
    */
   public FormatInfoModel getChangeFormat() {
      return changeFormat;
   }

   public void setChangeFormat(FormatInfoModel changeFormat) {
      this.changeFormat = changeFormat;
   }

   /**
    * @return the format of the percent change badge.
    */
   public FormatInfoModel getPercentFormat() {
      return percentFormat;
   }

   public void setPercentFormat(FormatInfoModel percentFormat) {
      this.percentFormat = percentFormat;
   }

   private String name;
   private String label;
   private String changeValue;
   private String percentValue;
   private FormatInfoModel changeFormat;
   private FormatInfoModel percentFormat;
}
