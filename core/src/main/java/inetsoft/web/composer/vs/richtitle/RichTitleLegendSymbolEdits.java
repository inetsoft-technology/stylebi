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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.Serializable;
import java.util.List;

/**
 * The author's unsaved legend symbol settings and the legends they are for.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RichTitleLegendSymbolEdits implements Serializable {
   /**
    * @return the legends the title's legend draws from.
    */
   public List<RichTitleLegendRef> getLegends() {
      return legends;
   }

   public void setLegends(List<RichTitleLegendRef> legends) {
      this.legends = legends;
   }

   /**
    * @return the symbol size the author set, or null if not changed.
    */
   public Integer getSymbolSize() {
      return symbolSize;
   }

   public void setSymbolSize(Integer symbolSize) {
      this.symbolSize = symbolSize;
   }

   /**
    * @return true if the author chose round corners, false if square, or null if not changed.
    */
   public Boolean getSymbolRoundCorners() {
      return symbolRoundCorners;
   }

   public void setSymbolRoundCorners(Boolean symbolRoundCorners) {
      this.symbolRoundCorners = symbolRoundCorners;
   }

   /**
    * @return true if the author chose the dot, or null if not changed.
    */
   public Boolean getSymbolDot() {
      return symbolDot;
   }

   public void setSymbolDot(Boolean symbolDot) {
      this.symbolDot = symbolDot;
   }

   /**
    * @return true if no value is set.
    */
   @JsonIgnore
   public boolean isEmpty() {
      return symbolSize == null && symbolRoundCorners == null && symbolDot == null;
   }

   private List<RichTitleLegendRef> legends;
   private Integer symbolSize;
   private Boolean symbolRoundCorners;
   private Boolean symbolDot;
}
