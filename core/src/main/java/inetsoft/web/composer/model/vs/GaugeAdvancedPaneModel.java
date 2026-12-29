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

import java.io.Serializable;

/**
 * Data transfer object that represents the {@link GaugePropertyDialogModel} for the
 * gauge property dialog
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class GaugeAdvancedPaneModel implements Serializable {
   public RangePaneModel getRangePaneModel() {
      if(rangePaneModel == null) {
         rangePaneModel = new RangePaneModel();
      }

      return rangePaneModel;
   }

   public void setRangePaneModel(
      RangePaneModel rangePaneModel)
   {
      this.rangePaneModel = rangePaneModel;
   }

   public boolean isShowValue() {
      return showValue;
   }

   public void setShowValue(boolean showValue) {
      this.showValue = showValue;
   }

   /** Whether the end marker (the dot at the end of the value) is shown on the modern faces. */
   public boolean isShowMarker() {
      return showMarker;
   }

   public void setShowMarker(boolean showMarker) {
      this.showMarker = showMarker;
   }

   /** The target line colour as #rrggbb, or null for the face's default. */
   public String getTargetColor() {
      return targetColor;
   }

   public void setTargetColor(String targetColor) {
      this.targetColor = targetColor;
   }

   /** A variable or expression target colour, carried through the dialog like the caption's. */
   public String getTargetColorRaw() {
      return targetColorRaw;
   }

   public void setTargetColorRaw(String targetColorRaw) {
      this.targetColorRaw = targetColorRaw;
   }

   public boolean isShowRangeBand() {
      return showRangeBand;
   }

   public void setShowRangeBand(boolean showRangeBand) {
      this.showRangeBand = showRangeBand;
   }

   public String getCaption() {
      return caption;
   }

   public void setCaption(String caption) {
      this.caption = caption;
   }

   public String getCaptionColor() {
      return captionColor;
   }

   public void setCaptionColor(String captionColor) {
      this.captionColor = captionColor;
   }

   public String getCaptionFontFamily() {
      return captionFontFamily;
   }

   public void setCaptionFontFamily(String captionFontFamily) {
      this.captionFontFamily = captionFontFamily;
   }

   /** The caption font size in pixels; 0 uses the face's default size. */
   public int getCaptionFontSize() {
      return captionFontSize;
   }

   public void setCaptionFontSize(int captionFontSize) {
      this.captionFontSize = captionFontSize;
   }

   public boolean isCaptionBold() {
      return captionBold;
   }

   public void setCaptionBold(boolean captionBold) {
      this.captionBold = captionBold;
   }

   public boolean isCaptionItalic() {
      return captionItalic;
   }

   public void setCaptionItalic(boolean captionItalic) {
      this.captionItalic = captionItalic;
   }

   /**
    * The design caption colour when it is not a plain colour (a variable or expression), carried
    * through the dialog so saving it does not erase it. Null when the colour is a plain one.
    */
   public String getCaptionColorRaw() {
      return captionColorRaw;
   }

   public void setCaptionColorRaw(String captionColorRaw) {
      this.captionColorRaw = captionColorRaw;
   }

   /** The design caption font when the font fields cannot express it; carried like the colour. */
   public String getCaptionFontRaw() {
      return captionFontRaw;
   }

   public void setCaptionFontRaw(String captionFontRaw) {
      this.captionFontRaw = captionFontRaw;
   }

   @Override
   public String toString() {
      return "GaugeAdvancedPaneModel{" +
         "rangePaneModel=" + rangePaneModel +
         '}';
   }

   private RangePaneModel rangePaneModel;
   private boolean showValue;
   private boolean showMarker = true;
   private String targetColor;
   private String targetColorRaw;
   private boolean showRangeBand = true;
   private String caption;
   private String captionColor;
   private String captionFontFamily;
   private int captionFontSize;
   private boolean captionBold;
   private boolean captionItalic;
   private String captionColorRaw;
   private String captionFontRaw;
}