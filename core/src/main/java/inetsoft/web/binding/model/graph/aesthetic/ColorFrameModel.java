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
package inetsoft.web.binding.model.graph.aesthetic;

import inetsoft.graph.rgb.SplineColorFrame;
import inetsoft.uql.viewsheet.graph.aesthetic.ColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearColorFrameWrapper;

public abstract class ColorFrameModel extends VisualFrameModel {
   public ColorFrameModel() {
   }

   public ColorFrameModel(ColorFrameWrapper wrapper) {
      super(wrapper);
      // only a spline ramp carries the author's pick
      setChanged(wrapper.isChanged() ||
                 wrapper instanceof LinearColorFrameWrapper ramp && ramp.isAuthorRamp() &&
                 ramp.getVisualFrame() instanceof SplineColorFrame);
   }

   /**
    * Check whether a dark contour draws this chart-level Teal in reverse.
    */
   public boolean isDarkDirection() {
      return darkDirection;
   }

   /**
    * Set whether a dark contour draws this chart-level Teal in reverse.
    */
   public void setDarkDirection(boolean darkDirection) {
      this.darkDirection = darkDirection;
   }

   private boolean darkDirection;
}
