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

import java.awt.*;
import java.io.Serializable;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SizePositionPaneModel implements Serializable {
   public int getTop() {
      return top;
   }

   public void setTop(int top) {
      this.top = top;
   }

   public int getLeft() {
      return left;
   }

   public void setLeft(int left) {
      this.left = left;
   }

   public int getWidth() {
      return width;
   }

   public void setWidth(int width) {
      this.width = width;
   }

   public int getHeight() {
      return height;
   }

   public void setHeight(int height) {
      this.height = height;
   }

   public int getTitleHeight() {
      return titleHeight;
   }

   public void setTitleHeight(int titleHeight) {
      this.titleHeight = titleHeight;
   }

   public int getCellHeight() {
      return cellHeight;
   }

   public void setCellHeight(int cellHeight) {
      this.cellHeight = cellHeight;
   }

   public Boolean getTitleHeightFollowsDensity() {
      return titleHeightFollowsDensity;
   }

   public void setTitleHeightFollowsDensity(Boolean titleHeightFollowsDensity) {
      this.titleHeightFollowsDensity = titleHeightFollowsDensity;
   }

   public Boolean getSizeFollowsDensity() {
      return sizeFollowsDensity;
   }

   public void setSizeFollowsDensity(Boolean sizeFollowsDensity) {
      this.sizeFollowsDensity = sizeFollowsDensity;
   }

   public boolean isDensityHeightOnly() {
      return densityHeightOnly;
   }

   public void setDensityHeightOnly(boolean densityHeightOnly) {
      this.densityHeightOnly = densityHeightOnly;
   }

   public Boolean getCellHeightFollowsDensity() {
      return cellHeightFollowsDensity;
   }

   public void setCellHeightFollowsDensity(Boolean cellHeightFollowsDensity) {
      this.cellHeightFollowsDensity = cellHeightFollowsDensity;
   }

   public boolean isContainer() {
      return container;
   }

   public void setContainer(boolean container) {
      this.container = container;
   }

   public boolean isLocked() {
      return locked;
   }

   public void setLocked(boolean locked) {
      this.locked = locked;
   }

   public void setPositions(Point pos, Dimension size) {
      Objects.requireNonNull(pos, "Assembly position must be non-null");
      Objects.requireNonNull(size, "Assembly size must be non-null");

      left = pos.x;
      top = pos.y;
      width = size.width;
      height = size.height;
   }

   public boolean isScaleVertical() {
      return scaleVertical;
   }

   public void setScaleVertical(boolean scaleVertical) {
      this.scaleVertical = scaleVertical;
   }

   /**
    * True for a KPI card, else null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Boolean getCard() {
      return card;
   }

   public void setCard(Boolean card) {
      this.card = card;
   }

   private int top;
   private Boolean card;
   private int left;
   private int width;
   private int height;
   private int titleHeight;
   private int cellHeight;
   // null: the assembly type does not follow the density row, so no control is offered
   private Boolean titleHeightFollowsDensity;
   private Boolean cellHeightFollowsDensity;
   private Boolean sizeFollowsDensity;
   private boolean densityHeightOnly;
   private boolean container;
   private boolean locked = false;
   private boolean scaleVertical = false;
}
