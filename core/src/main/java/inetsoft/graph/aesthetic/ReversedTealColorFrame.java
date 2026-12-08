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
package inetsoft.graph.aesthetic;

/**
 * The shipped Teal stops in reverse order, dark to light, so a dark contour draws its densest
 * level in the palest stop. Render only: it is never stored, and the chart keeps its Teal.
 *
 * @version 15.0
 * @author InetSoft Technology
 */
public class ReversedTealColorFrame extends TealColorFrame {
   /**
    * Create a frame with the field, legend spec, scale option and scale of a Teal.
    */
   public static ReversedTealColorFrame from(TealColorFrame teal) {
      ReversedTealColorFrame frame = new ReversedTealColorFrame();
      frame.setField(teal.getField());
      frame.setLegendSpec(teal.getLegendSpec());
      frame.setScaleOption(teal.getScaleOption());

      if(teal.getScale() != null) {
         frame.setScale(teal.getScale().clone());
      }

      return frame;
   }

   @Override
   protected String[] getColorRamps() {
      String stops = super.getColorRamps()[0];
      StringBuilder reversed = new StringBuilder(stops.length());

      for(int i = stops.length() - 6; i >= 0; i -= 6) {
         reversed.append(stops, i, i + 6);
      }

      return new String[] { reversed.toString() };
   }

   private static final long serialVersionUID = 1L;
}
