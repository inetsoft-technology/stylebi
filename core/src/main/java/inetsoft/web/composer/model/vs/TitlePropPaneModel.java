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
package inetsoft.web.composer.model.vs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbolEdits;

import java.io.Serializable;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TitlePropPaneModel implements Serializable {
   public boolean isVisible() {
      return visible;
   }

   public void setVisible(boolean visible) {
      this.visible = visible;
   }

   public String getTitle() {
      return title;
   }

   public void setTitle(String title) {
      this.title = title;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public RichTitleDraft getRichTitle() {
      return richTitle;
   }

   public void setRichTitle(RichTitleDraft richTitle) {
      this.richTitle = richTitle;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Boolean getRichTitleMarked() {
      return richTitleMarked;
   }

   public void setRichTitleMarked(Boolean richTitleMarked) {
      this.richTitleMarked = richTitleMarked;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getFlatTitle() {
      return flatTitle;
   }

   public void setFlatTitle(String flatTitle) {
      this.flatTitle = flatTitle;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Boolean getHideColorLegend() {
      return hideColorLegend;
   }

   public void setHideColorLegend(Boolean hideColorLegend) {
      this.hideColorLegend = hideColorLegend;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Boolean getScriptSetsTitle() {
      return scriptSetsTitle;
   }

   public void setScriptSetsTitle(Boolean scriptSetsTitle) {
      this.scriptSetsTitle = scriptSetsTitle;
   }

   @JsonInclude(JsonInclude.Include.NON_EMPTY)
   public List<String> getScriptRunNames() {
      return scriptRunNames;
   }

   public void setScriptRunNames(List<String> scriptRunNames) {
      this.scriptRunNames = scriptRunNames;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public RichTitleLegendSymbolEdits getLegendSymbols() {
      return legendSymbols;
   }

   public void setLegendSymbols(RichTitleLegendSymbolEdits legendSymbols) {
      this.legendSymbols = legendSymbols;
   }

   private RichTitleLegendSymbolEdits legendSymbols;
   private boolean visible;
   private Boolean scriptSetsTitle;
   private List<String> scriptRunNames;
   private String title;
   private RichTitleDraft richTitle;
   private Boolean richTitleMarked;
   private String flatTitle;
   private Boolean hideColorLegend;
}
