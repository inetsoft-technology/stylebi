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
package inetsoft.web.composer.vs.kpicard;

import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.web.viewsheet.model.*;

import java.awt.Dimension;

/**
 * A card with unsaved settings, as the viewer would draw it. What it doesn't have is left out.
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
public class KpiCardPreviewModel {
   public KpiCardPreviewModel() {
   }

   /**
    * @param size the size the card gets when it is saved.
    * @param card the model the viewer draws the card from.
    */
   public KpiCardPreviewModel(Dimension size, VSTextModel card) {
      width = size.width;
      height = size.height;
      format = card.getObjectFormat();
      look = card.getCardLook();
      title = card.getRichTitle();
      spoken = card.getRichTitleSpoken();
      unmarkedText = look == null ? card.getText() : null;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   /**
    * @return the format of the object, with the fill of the card.
    */
   public VSFormatModel getFormat() {
      return format;
   }

   public VSKpiCardLookModel getLook() {
      return look;
   }

   public ResolvedRichTitle getTitle() {
      return title;
   }

   /**
    * @return what a screen reader says for the card.
    */
   public String getSpoken() {
      return spoken;
   }

   /**
    * @return the color behind the card, that of the dashboard.
    */
   public String getBackdrop() {
      return backdrop;
   }

   public void setBackdrop(String backdrop) {
      this.backdrop = backdrop;
   }

   /**
    * @return the plain text of a card that isn't drawn as one, else null.
    */
   public String getUnmarkedText() {
      return unmarkedText;
   }

   /**
    * @return why something of the card is missing, or null.
    */
   public String getError() {
      return error;
   }

   public void setError(String error) {
      this.error = error;
   }

   /**
    * @return true if the values are read from the first of several rows.
    */
   public boolean isMoreRows() {
      return moreRows;
   }

   public void setMoreRows(boolean moreRows) {
      this.moreRows = moreRows;
   }

   /**
    * @return true if a read of the data reached its row limit.
    */
   public boolean isLimited() {
      return limited;
   }

   public void setLimited(boolean limited) {
      this.limited = limited;
   }

   /**
    * @return what the card has too little of to draw its trend, or null when the trend is drawn
    *         or is missing for another reason.
    */
   public TrendRoom getTrendRoom() {
      return trendRoom;
   }

   public void setTrendRoom(TrendRoom trendRoom) {
      this.trendRoom = trendRoom;
   }

   public enum TrendRoom {
      WIDTH, HEIGHT
   }

   private int width;
   private int height;
   private VSFormatModel format;
   private VSKpiCardLookModel look;
   private ResolvedRichTitle title;
   private String spoken;
   private String backdrop;
   private String unmarkedText;
   private String error;
   private boolean moreRows;
   private boolean limited;
   private TrendRoom trendRoom;
}
