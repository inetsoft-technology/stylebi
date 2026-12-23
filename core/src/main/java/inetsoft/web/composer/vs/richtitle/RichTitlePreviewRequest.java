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

/**
 * A draft to preview, with the unsaved chart settings that replace the stored ones.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RichTitlePreviewRequest implements Serializable {
   public RichTitleDraft getDraft() {
      return draft;
   }

   public void setDraft(RichTitleDraft draft) {
      this.draft = draft;
   }

   /**
    * @return the chart width to use, or null for the stored one.
    */
   public Integer getWidth() {
      return width;
   }

   public void setWidth(Integer width) {
      this.width = width;
   }

   /**
    * @return the chart padding to use, or null for the stored one.
    */
   public RichTitleDraft.Padding getPadding() {
      return padding;
   }

   public void setPadding(RichTitleDraft.Padding padding) {
      this.padding = padding;
   }

   /**
    * @return whether the author sets the title height, or null for the stored setting.
    */
   public Boolean getUserTitleHeight() {
      return userTitleHeight;
   }

   public void setUserTitleHeight(Boolean userTitleHeight) {
      this.userTitleHeight = userTitleHeight;
   }

   /**
    * @return the author's title height, or null for the stored one.
    */
   public Integer getTitleHeight() {
      return titleHeight;
   }

   public void setTitleHeight(Integer titleHeight) {
      this.titleHeight = titleHeight;
   }

   /**
    * @return whether the dialog opened on a plain title, or null to read the stored title.
    */
   public Boolean getOpenedPlain() {
      return openedPlain;
   }

   public void setOpenedPlain(Boolean openedPlain) {
      this.openedPlain = openedPlain;
   }

   /**
    * @return the unsaved legend symbol edits to draw, or null for none.
    */
   public RichTitleLegendSymbolEdits getLegendSymbols() {
      return legendSymbols;
   }

   public void setLegendSymbols(RichTitleLegendSymbolEdits legendSymbols) {
      this.legendSymbols = legendSymbols;
   }

   /**
    * @return true if the draft is the chart's footer.
    */
   public boolean isFooter() {
      return footer;
   }

   public void setFooter(boolean footer) {
      this.footer = footer;
   }

   /**
    * @return the chart height to use, or null for the stored one.
    */
   public Integer getHeight() {
      return height;
   }

   public void setHeight(Integer height) {
      this.height = height;
   }

   /**
    * @return whether the chart shows its title, or null for the stored setting.
    */
   public Boolean getTitleVisible() {
      return titleVisible;
   }

   public void setTitleVisible(Boolean titleVisible) {
      this.titleVisible = titleVisible;
   }

   private RichTitleDraft draft;
   private boolean footer;
   private Integer height;
   private Boolean titleVisible;
   private RichTitleLegendSymbolEdits legendSymbols;
   private Integer width;
   private RichTitleDraft.Padding padding;
   private Boolean userTitleHeight;
   private Integer titleHeight;
   private Boolean openedPlain;
}
