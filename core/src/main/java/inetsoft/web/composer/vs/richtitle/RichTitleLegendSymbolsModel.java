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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.io.Serializable;
import java.util.List;

/**
 * The legends a title's legend draws from and the first one's stored symbol settings.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RichTitleLegendSymbolsModel implements Serializable {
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
    * @return the first legend's stored symbol size.
    */
   public int getSymbolSize() {
      return symbolSize;
   }

   public void setSymbolSize(int symbolSize) {
      this.symbolSize = symbolSize;
   }

   private List<RichTitleLegendRef> legends;
   private int symbolSize;
}
