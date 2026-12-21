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
 * What the preview found for one cell box that has rules: its matched rule and its driver.
 */
public class RichTitleBoxPreview implements Serializable {
   public RichTitleBoxPreview() {
   }

   public RichTitleBoxPreview(int row, int col, String match, String driverType,
                              String driverText)
   {
      this.row = row;
      this.col = col;
      this.match = match;
      this.driverType = driverType;
      this.driverText = driverText;
   }

   public int getRow() {
      return row;
   }

   public void setRow(int row) {
      this.row = row;
   }

   public int getCol() {
      return col;
   }

   public void setCol(int col) {
      this.col = col;
   }

   /**
    * @return the name of the matched rule, or null for none.
    */
   public String getMatch() {
      return match;
   }

   public void setMatch(String match) {
      this.match = match;
   }

   /**
    * @return the type the condition dialog offers for the driver.
    */
   public String getDriverType() {
      return driverType;
   }

   public void setDriverType(String driverType) {
      this.driverType = driverType;
   }

   /**
    * @return the driver as text, or null when it is empty.
    */
   public String getDriverText() {
      return driverText;
   }

   public void setDriverText(String driverText) {
      this.driverText = driverText;
   }

   private int row;
   private int col;
   private String match;
   private String driverType;
   private String driverText;
}
